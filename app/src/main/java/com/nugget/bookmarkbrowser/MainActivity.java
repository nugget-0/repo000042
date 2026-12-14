package com.nugget.bookmarkbrowser;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {

    private static final int FILE_REQ = 42;
    private static final String DEFAULT_HOME = "https://www.google.com";

    private WebView web;
    private EditText urlBar;
    private ProgressBar progress;
    private FrameLayout root;
    private SharedPreferences prefs;
    private ValueCallback<Uri[]> fileCallback;
    private View fullscreenView;
    private WebChromeClient.CustomViewCallback fullscreenCallback;
    private WebChromeClient chrome;

    // ---------------------------------------------------------------- setup

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("nugget_marks", MODE_PRIVATE);
        getWindow().setStatusBarColor(Color.parseColor("#111111"));
        buildUi();
        setupWebView();

        Uri data = getIntent() != null ? getIntent().getData() : null;
        if (data != null) go(data.toString());
        else go(prefs.getString("home", DEFAULT_HOME));
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent != null && intent.getData() != null) go(intent.getData().toString());
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private TextView barButton(String label, View.OnClickListener click) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextColor(Color.parseColor("#FFC83D"));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        b.setGravity(Gravity.CENTER);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(42), dp(44)));
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true);
        b.setBackgroundResource(tv.resourceId);
        b.setOnClickListener(click);
        return b;
    }

    private void buildUi() {
        root = new FrameLayout(this);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Color.parseColor("#111111"));
        bar.setPadding(dp(4), dp(4), dp(4), dp(4));

        bar.addView(barButton("←", v -> { if (web.canGoBack()) web.goBack(); }));

        urlBar = new EditText(this);
        urlBar.setSingleLine(true);
        urlBar.setInputType(InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_CLASS_TEXT);
        urlBar.setImeOptions(EditorInfo.IME_ACTION_GO);
        urlBar.setSelectAllOnFocus(true);
        urlBar.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        urlBar.setTextColor(Color.WHITE);
        urlBar.setHintTextColor(Color.parseColor("#888888"));
        urlBar.setHint("Search, URL or javascript:");
        urlBar.setPadding(dp(12), dp(6), dp(12), dp(6));
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(Color.parseColor("#2A2A2A"));
        pill.setCornerRadius(dp(20));
        urlBar.setBackground(pill);
        LinearLayout.LayoutParams urlLp = new LinearLayout.LayoutParams(0, dp(40), 1f);
        urlLp.setMargins(dp(4), 0, dp(4), 0);
        urlBar.setLayoutParams(urlLp);
        urlBar.setOnEditorActionListener((v, actionId, event) -> {
            boolean enter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_DOWN;
            if (actionId == EditorInfo.IME_ACTION_GO || enter) {
                go(urlBar.getText().toString());
                hideKeyboard();
                return true;
            }
            return false;
        });
        bar.addView(urlBar);

        bar.addView(barButton("⟳", v -> web.reload()));
        bar.addView(barButton("★", v -> showBookmarks()));
        bar.addView(barButton("⋮", this::showMenu));

        column.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#FFC83D")));
        column.addView(progress, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));

        web = new WebView(this);
        column.addView(web, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(column, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
    }

    private void setupWebView() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportMultipleWindows(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);

        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                String lower = url.toLowerCase();
                if (lower.startsWith("http:") || lower.startsWith("https:") || lower.startsWith("about:")
                        || lower.startsWith("data:") || lower.startsWith("blob:") || lower.startsWith("file:")) {
                    return false;
                }
                if (lower.startsWith("javascript:")) {
                    runBookmarklet(url);
                    return true;
                }
                // intent:, mailto:, tel:, market: etc → hand to other apps
                try {
                    Intent i = lower.startsWith("intent:")
                            ? Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
                            : new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                    startActivity(i);
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "No app can open that link", Toast.LENGTH_SHORT).show();
                }
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                if (!urlBar.hasFocus()) urlBar.setText(url);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (!urlBar.hasFocus()) urlBar.setText(url);
                CookieManager.getInstance().flush();
            }
        });

        chrome = new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int p) {
                progress.setProgress(p);
                progress.setVisibility(p >= 100 ? View.INVISIBLE : View.VISIBLE);
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = cb;
                try {
                    startActivityForResult(params.createIntent(), FILE_REQ);
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (fullscreenView != null) { callback.onCustomViewHidden(); return; }
                fullscreenView = view;
                fullscreenCallback = callback;
                fullscreenView.setBackgroundColor(Color.BLACK);
                root.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            }

            @Override
            public void onHideCustomView() {
                if (fullscreenView == null) return;
                root.removeView(fullscreenView);
                fullscreenView = null;
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
                if (fullscreenCallback != null) fullscreenCallback.onCustomViewHidden();
                fullscreenCallback = null;
            }
        };
        web.setWebChromeClient(chrome);

        web.setDownloadListener((url, userAgent, contentDisposition, mimeType, length) -> {
            try {
                String name = URLUtil.guessFileName(url, contentDisposition, mimeType);
                DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
                r.setMimeType(mimeType);
                String cookies = CookieManager.getInstance().getCookie(url);
                if (cookies != null) r.addRequestHeader("Cookie", cookies);
                r.addRequestHeader("User-Agent", userAgent);
                r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
                ((DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE)).enqueue(r);
                Toast.makeText(this, "Downloading " + name, Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Exception ignored) {
                    Toast.makeText(this, "Can't download that", Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    // ---------------------------------------------------------------- navigation

    private void go(String input) {
        String t = input == null ? "" : input.trim();
        if (t.isEmpty()) return;
        String lower = t.toLowerCase();
        if (lower.startsWith("javascript:")) {
            runBookmarklet(t);
            return;
        }
        String url;
        if (lower.matches("^[a-z][a-z0-9+.-]*:.*") && !lower.startsWith("localhost") && !lower.matches("^[^/]+\\.[a-z]{2,}:\\d+.*")) {
            url = t; // already has a scheme (https:, about:, data:, file: ...)
        } else if (!t.contains(" ") && (t.contains(".") || lower.startsWith("localhost"))) {
            url = "https://" + t;
        } else {
            url = "https://www.google.com/search?q=" + Uri.encode(t);
        }
        web.loadUrl(url);
        urlBar.setText(url);
        web.requestFocus();
    }

    /** Runs a javascript: bookmarklet on the current page, like a desktop browser does. */
    private void runBookmarklet(String bookmarklet) {
        String code = bookmarklet.trim().substring("javascript:".length());
        code = percentDecode(code);
        if (code.trim().isEmpty()) return;
        web.evaluateJavascript(code, null);
        urlBar.clearFocus();
        urlBar.setText(web.getUrl());
        hideKeyboard();
    }

    /** Decodes %XX escapes like browsers do for javascript: URLs, leaving broken ones (like a%b) alone. */
    static String percentDecode(String s) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int i = 0, n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (c == '%' && i + 2 < n && hex(s.charAt(i + 1)) >= 0 && hex(s.charAt(i + 2)) >= 0) {
                out.write(hex(s.charAt(i + 1)) * 16 + hex(s.charAt(i + 2)));
                i += 3;
            } else {
                int cp = s.codePointAt(i);
                byte[] b = new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8);
                out.write(b, 0, b.length);
                i += Character.charCount(cp);
            }
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static int hex(char c) {
        if (c >= '0' && c <= '9') return c - '0';
        if (c >= 'a' && c <= 'f') return c - 'a' + 10;
        if (c >= 'A' && c <= 'F') return c - 'A' + 10;
        return -1;
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(urlBar.getWindowToken(), 0);
        urlBar.clearFocus();
    }

    @Override
    public void onBackPressed() {
        if (fullscreenView != null) {
            chrome.onHideCustomView();
        } else if (web.canGoBack()) {
            web.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == FILE_REQ && fileCallback != null) {
            fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data));
            fileCallback = null;
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        CookieManager.getInstance().flush();
    }

    // ---------------------------------------------------------------- bookmarks

    private JSONArray loadMarks() {
        try {
            return new JSONArray(prefs.getString("marks", "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private void saveMarks(JSONArray a) {
        prefs.edit().putString("marks", a.toString()).apply();
    }

    private static boolean isBookmarklet(String url) {
        return url.trim().toLowerCase().startsWith("javascript:");
    }

    private void showBookmarks() {
        final JSONArray marks = loadMarks();
        if (marks.length() == 0) {
            new AlertDialog.Builder(this)
                    .setTitle("Bookmarks")
                    .setMessage("No bookmarks yet.\n\nTap ⋮ → \"New bookmarklet\" to paste one in, or ⋮ → \"Bookmark this page\".")
                    .setPositiveButton("New bookmarklet", (d, w) -> editMark(-1, "", "javascript:"))
                    .setNegativeButton("Close", null)
                    .show();
            return;
        }
        String[] labels = new String[marks.length()];
        for (int i = 0; i < marks.length(); i++) {
            JSONObject m = marks.optJSONObject(i);
            String name = m == null ? "?" : m.optString("name", "?");
            String url = m == null ? "" : m.optString("url", "");
            labels[i] = (isBookmarklet(url) ? "⚡ " : "🔖 ") + name;
        }
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Bookmarks  (hold one to edit)")
                .setItems(labels, (d, which) -> {
                    JSONObject m = marks.optJSONObject(which);
                    if (m != null) go(m.optString("url"));
                })
                .setPositiveButton("New bookmarklet", (d, w) -> editMark(-1, "", "javascript:"))
                .setNegativeButton("Close", null)
                .create();
        dialog.show();
        dialog.getListView().setOnItemLongClickListener((AdapterView<?> parent, View view, int pos, long id) -> {
            dialog.dismiss();
            markOptions(pos);
            return true;
        });
    }

    private void markOptions(int index) {
        JSONArray marks = loadMarks();
        JSONObject m = marks.optJSONObject(index);
        if (m == null) return;
        String name = m.optString("name");
        String url = m.optString("url");
        new AlertDialog.Builder(this)
                .setTitle(name)
                .setItems(new String[]{"Edit", "Copy code / URL", "Move to top", "Delete"}, (d, which) -> {
                    if (which == 0) {
                        editMark(index, name, url);
                    } else if (which == 1) {
                        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                        cm.setPrimaryClip(ClipData.newPlainText(name, url));
                        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show();
                    } else if (which == 2) {
                        JSONArray a = loadMarks();
                        JSONArray b = new JSONArray();
                        b.put(a.optJSONObject(index));
                        for (int i = 0; i < a.length(); i++) if (i != index) b.put(a.optJSONObject(i));
                        saveMarks(b);
                        showBookmarks();
                    } else {
                        new AlertDialog.Builder(this)
                                .setMessage("Delete \"" + name + "\"?")
                                .setPositiveButton("Delete", (d2, w2) -> {
                                    JSONArray a = loadMarks();
                                    JSONArray b = new JSONArray();
                                    for (int i = 0; i < a.length(); i++) if (i != index) b.put(a.optJSONObject(i));
                                    saveMarks(b);
                                    showBookmarks();
                                })
                                .setNegativeButton("Cancel", null)
                                .show();
                    }
                })
                .show();
    }

    /** index -1 = new bookmark. No length limit, so huge bookmarklets fit. */
    private void editMark(int index, String name, String url) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);

        EditText nameIn = new EditText(this);
        nameIn.setHint("Name");
        nameIn.setSingleLine(true);
        nameIn.setText(name);
        box.addView(nameIn);

        EditText urlIn = new EditText(this);
        urlIn.setHint("URL or javascript:...");
        urlIn.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        urlIn.setMinLines(3);
        urlIn.setMaxLines(8);
        urlIn.setGravity(Gravity.TOP | Gravity.START);
        urlIn.setTypeface(Typeface.MONOSPACE);
        urlIn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        urlIn.setText(url);
        box.addView(urlIn);

        new AlertDialog.Builder(this)
                .setTitle(index < 0 ? "New bookmark" : "Edit bookmark")
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    String n = nameIn.getText().toString().trim();
                    String u = urlIn.getText().toString().trim();
                    if (u.isEmpty() || u.equalsIgnoreCase("javascript:")) {
                        Toast.makeText(this, "Nothing to save", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (n.isEmpty()) n = isBookmarklet(u) ? "Bookmarklet" : u;
                    try {
                        JSONObject o = new JSONObject();
                        o.put("name", n);
                        o.put("url", u);
                        JSONArray a = loadMarks();
                        if (index < 0) a.put(o);
                        else a.put(index, o);
                        saveMarks(a);
                        Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
                    } catch (Exception e) {
                        Toast.makeText(this, "Couldn't save", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ---------------------------------------------------------------- menu

    private void showMenu(View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        Menu m = pm.getMenu();
        m.add(0, 1, 0, "Forward");
        m.add(0, 2, 0, "Home");
        m.add(0, 3, 0, "Bookmark this page");
        m.add(0, 4, 0, "New bookmarklet");
        m.add(0, 5, 0, "Run bookmarklet from clipboard");
        m.add(0, 6, 0, "Share page");
        m.add(0, 7, 0, "Set this page as home");
        m.add(0, 8, 0, "Clear cookies & site data");
        pm.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    if (web.canGoForward()) web.goForward();
                    break;
                case 2:
                    go(prefs.getString("home", DEFAULT_HOME));
                    break;
                case 3:
                    editMark(-1, web.getTitle() == null ? "" : web.getTitle(), web.getUrl() == null ? "" : web.getUrl());
                    break;
                case 4:
                    editMark(-1, "", "javascript:");
                    break;
                case 5: {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    CharSequence clip = null;
                    if (cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                        clip = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
                    }
                    if (clip == null || clip.toString().trim().isEmpty()) {
                        Toast.makeText(this, "Clipboard is empty", Toast.LENGTH_SHORT).show();
                    } else {
                        String c = clip.toString().trim();
                        // also accepts plain JS without the javascript: part
                        runBookmarklet(isBookmarklet(c) ? c : "javascript:" + c.replace("%", "%25"));
                    }
                    break;
                }
                case 6: {
                    Intent i = new Intent(Intent.ACTION_SEND);
                    i.setType("text/plain");
                    i.putExtra(Intent.EXTRA_TEXT, web.getUrl());
                    startActivity(Intent.createChooser(i, "Share"));
                    break;
                }
                case 7:
                    if (web.getUrl() != null) {
                        prefs.edit().putString("home", web.getUrl()).apply();
                        Toast.makeText(this, "Home set", Toast.LENGTH_SHORT).show();
                    }
                    break;
                case 8:
                    new AlertDialog.Builder(this)
                            .setMessage("Clear all cookies, logins and site storage? (Bookmarks stay.)")
                            .setPositiveButton("Clear", (d, w) -> {
                                CookieManager.getInstance().removeAllCookies(null);
                                android.webkit.WebStorage.getInstance().deleteAllData();
                                web.clearCache(true);
                                web.reload();
                            })
                            .setNegativeButton("Cancel", null)
                            .show();
                    break;
            }
            return true;
        });
        pm.show();
    }
}
